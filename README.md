<p align="center">
  <img src="docs/images/velune.png" alt="" width="88">
</p>

<h1 align="center">Velune</h1>
<p align="center"><strong>打开就看直播，错过的节目往上找。</strong></p>
<p align="center">Android TV · Google TV　 /　 30 个频道　 /　 正式版 1.1.0</p>
<p align="center">
  <a href="https://github.com/Hv-vH/ZTV/releases/download/v1.1.0/Velune-1.1.0.apk"><strong>下载正式版 APK</strong></a>　·　
  <a href="#开始观看">开始观看</a>　·　
  <a href="docs/REMOTE.md">遥控器与台号</a>　·　
  <a href="docs/PERFORMANCE.md">实机测量</a>　·　
  <a href="CHANGELOG.md">版本记录</a>　·　
  <a href="docs/DEVELOPMENT.md">参与开发</a>
</p>

![电视实机上的央视节目单，左侧选台，右侧浏览时段，连接直播时右上角保留频道封面](docs/images/guide-motion.jpg)

Velune 原名「新蓝 TV」，把[浙江广电](https://www.cztv.com/liveTV/106)和[央视网](https://tv.cctv.com/live/index.shtml)的直播与节目单放在一起。打开应用，直接回到上次成功播放的频道。按菜单键，画面缩到右上角，浏览其他频道时声音和画面继续播放。

**1.1 新增**　按菜单时，直播画面平滑缩入小窗。再按一次就能中途折返。焦点跟随方向键滑动，日期和画质从对应按钮展开。[查看界面与动效](docs/UI_DESIGN.md) · [实机测量](docs/PERFORMANCE.md)

| 观看方式 | 浙江 · 01–10 | 央视 · 11–30 |
| --- | --- | --- |
| 看直播 | 10 个频道，沿用原有顺序 | 20 个频道，含体育赛事和中文国际三版 |
| 找节目 | 当天完整节目单，按播出时间自动更新 | 今天及前六天，按北京时间选日期 |
| 错过节目 | 确认后看该台直播 | 直播按左回退 30 秒，也可从节目单回看已结束的节目 |
| 选画质 | 跟随网页播放 | 显示当前页面提供的选项和实际画面分辨率 |

<p align="center">
  <img src="docs/images/zhejiang.jpg" width="49%" alt="浙江频道的晨雾江面">
  <img src="docs/images/cctv.jpg" width="49%" alt="央视频道的城市暮色">
</p>

## 开始观看

需要 Android TV 或 Google TV 设备、系统 API 23 及以上、可用的系统 WebView 和网络。首次打开默认播放 **05 民生休闲**。

[下载 Velune 1.1.0](https://github.com/Hv-vH/ZTV/releases/download/v1.1.0/Velune-1.1.0.apk) · [核对 SHA-256](https://github.com/Hv-vH/ZTV/releases/download/v1.1.0/SHA256SUMS) · [发行说明](https://github.com/Hv-vH/ZTV/releases/tag/v1.1.0)

已安装同签名的 1.0.0 或 0.4.1 正式版时，可直接覆盖升级，保留上次观看的频道。早期调试版可能使用其他签名，安装前请看[升级说明](docs/RELEASE.md)。

1. **换台**　上下键切台，或直接输入频道号。输入 `24` 进入 CCTV‑13 新闻。
2. **看进度**　按 OK，焦点落在当前播放点。按下进入节目单、画质等选项，按上回到进度条。
3. **重看刚才的片段**　央视直播直接按左回退 30 秒，回看时左右键各跳 30 秒。浙江只支持直播，左右键会让进度点轻轻回弹。
4. **找一整档节目**　央视按「菜单 → 右 → 上 → OK」看上一档。在节目区按「右 → 上 → OK」可选其他日期。浙江同台确认节目会直接收起菜单。
5. **调画质**　央视直播按「OK → 下 → 右 → OK」。可选档位由网页提供。
6. **返回与退出**　返回键逐层收起面板，回看时再按一次回到直播。全屏直播按返回会询问是否退出，默认选择「继续观看」。

[完整按键与频道对照](docs/REMOTE.md) · [安装、签名与升级](docs/RELEASE.md) · [1.1.0 更新详情](docs/releases/v1.1.0.md)

> 节目、清晰度和回看范围由播出方决定。部分时段可能受版权、地区或播出安排限制。Velune 是独立客户端，与播出方没有隶属关系。应用使用官方网页播放，不提供节目下载或独立直播源。

## 从源码构建

安装 JDK 17、Android SDK Platform 36 和 Build Tools 35.0.0，配置 `ANDROID_HOME` 或 Android Studio 的 `local.properties`。Gradle Wrapper 已随仓库提供。

```sh
./gradlew :core:test :app:lintDebug :app:assembleDebug
node --test tools/*.test.mjs
python3 -m unittest discover -s tools -p 'test_*.py'
```

调试包位于 `app/build/outputs/apk/debug/app-debug.apk`，桌面名称为 **Velune Dev**。本地没有发布密钥也能构建和测试它。安装到已授权的指定设备时，将 `TV_SERIAL` 设为该设备的 ADB 序列号。

```sh
adb -s "$TV_SERIAL" install -r app/build/outputs/apk/debug/app-debug.apk
```

## 仓库导览

| 想了解什么 | 从这里开始 |
| --- | --- |
| 如何加频道、维护节目数据 | [核心模块](core/src/main/java/tv/ztv/core) · [架构与数据流](docs/DEVELOPMENT.md) |
| 如何处理预热、首帧、切台与回看 | [播放调度](app/src/main/java/com/example/cztvtv/PlaybackDeck.java) · [WebPlayer](app/src/main/java/com/example/cztvtv/WebPlayer.java) · [网页适配器](app/src/main/assets/player.js) |
| 电视上的布局与焦点 | [界面规范](docs/UI_DESIGN.md) · [标志、字体与素材](brand-spec.md) |
| 如何复现测试和性能数据 | [性能报告](docs/PERFORMANCE.md) · [测试工具](tools) |
| 反馈问题或提交改动 | [贡献指南](CONTRIBUTING.md) · [构建检查](.github/workflows/android.yml) |

## 隐私与内容

应用只声明网络权限。本机会记住最后成功播放的频道和最近观看的央视频道。节目单保存在进程内。在支持独立静音的设备上，看浙江直播时应用会提前加载一个央视网页，短暂使用额外流量和内存，准备好后暂停。应用退到后台会释放播放页面。

网页可按其自身策略使用 WebView 的缓存、Cookie 和站点存储。应用没有账户、独立统计服务或远程日志上传。提交问题时请移除个人信息、设备地址、完整网页请求和播放凭证。

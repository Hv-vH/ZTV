<p align="center">
  <img src="docs/images/velune.png" alt="" width="88">
</p>

<h1 align="center">Velune</h1>
<p align="center"><strong>打开就看直播，错过的节目往上找。</strong></p>
<p align="center">Android TV · Google TV　 /　 30 个频道　 /　 1.0.0 Beta 1</p>
<p align="center">
  <a href="https://github.com/Hv-vH/ZTV/releases">版本下载</a>　·　
  <a href="#开始观看">开始观看</a>　·　
  <a href="docs/REMOTE.md">遥控器与台号</a>　·　
  <a href="docs/PERFORMANCE.md">实机测量</a>　·　
  <a href="CHANGELOG.md">版本记录</a>　·　
  <a href="docs/DEVELOPMENT.md">参与开发</a>
</p>

![电视实机上的央视节目单，左侧选台，右侧浏览时段，右上保留当前画面](docs/images/guide.jpg)

Velune 是原「新蓝 TV」的下一版。它把[浙江广电](https://www.cztv.com/liveTV/106)和[央视网](https://tv.cctv.com/live/index.shtml)的直播与节目单放在一起。打开应用，直接回到上次成功播放的频道。按菜单键，画面缩到右上角，浏览其他频道时声音和画面继续播放。

| 观看方式 | 浙江 · 01–10 | 央视 · 11–30 |
| --- | --- | --- |
| 看直播 | 10 个频道，沿用原有顺序 | 20 个频道，含体育赛事和中文国际三版 |
| 找节目 | 当天完整节目单，按播出时间自动更新 | 今天及前六天，按北京时间选日期 |
| 错过节目 | 确认后看该台直播 | 已结束的节目可尝试回看、暂停、前后跳 30 秒 |
| 选画质 | 跟随网页播放 | 显示当前页面提供的选项和实际画面分辨率 |

<p align="center">
  <img src="docs/images/zhejiang.jpg" width="49%" alt="浙江频道的晨雾江面">
  <img src="docs/images/cctv.jpg" width="49%" alt="央视频道的城市暮色">
</p>

## 开始观看

需要 Android TV 或 Google TV 设备、系统 API 23 及以上、可用的系统 WebView 和网络。首次打开默认播放 **05 民生休闲**。

[Releases](https://github.com/Hv-vH/ZTV/releases) 列出已公开的安装包。已有旧调试版时建议先装文件名以 `-preview.apk` 结尾的独立预览版，保留原来的安装。开发分支可能早于公开版本，可按下方说明[从源码构建](#从源码构建)。

1. **换台**　上下键切台，或直接输入频道号。输入 `24` 进入 CCTV‑13 新闻。
2. **看刚才的节目**　按「菜单 → 右 → 上 → OK」。在央视节目单中，带回看标识的时段会从节目开始处播放。
3. **看昨天**　在央视节目单按「右 → 上 → OK」，选日期后再选节目。
4. **调画质**　在央视直播画面按「右 → OK」。可选档位由网页提供。回看时按 OK 打开控制栏。
5. **回到直播**　收起控制栏后按返回键。已经在看浙江频道时，确认同台节目只会关闭菜单。

[完整按键与频道对照](docs/REMOTE.md) · [安装、签名与升级](docs/RELEASE.md) · [Beta 1 说明](docs/releases/v1.0.0-beta.1.md)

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
| 如何处理首帧、切台、画质与回看 | [WebPlayer](app/src/main/java/com/example/cztvtv/WebPlayer.java) · [网页适配器](app/src/main/assets/player.js) |
| 电视上的布局与焦点 | [界面规范](docs/UI_DESIGN.md) · [标志、字体与素材](brand-spec.md) |
| 如何复现测试和性能数据 | [性能报告](docs/PERFORMANCE.md) · [测试工具](tools) |
| 反馈问题或提交改动 | [贡献指南](CONTRIBUTING.md) · [构建检查](.github/workflows/android.yml) |

## 隐私与内容

应用只声明网络权限。它在本机记住最后成功播放的频道，节目单保存在进程内。网页可按其自身策略使用 WebView 的缓存、Cookie 和站点存储。应用没有账户、独立统计服务或远程日志上传。提交问题时请移除个人信息、设备地址、完整网页请求和播放凭证。

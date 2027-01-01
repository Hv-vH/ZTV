# 开发指南

Velune 保留原应用 ID 与发布签名。Android 部分用 Java 17 编写。节目、时间与大部分状态转换放在纯 JVM 模块，单元测试无需联网或启动 WebView。电视只负责输入、绘制、生命周期和网页宿主。

## 环境与运行

| 工具 | 版本与用途 |
| --- | --- |
| JDK | 17 |
| Android | 最低 API 23，编译与目标 API 36，Build Tools 35.0.0 |
| Gradle | Wrapper 8.13，发行包 SHA‑256 已固定 |
| Android Gradle Plugin | 8.13.2 |
| Node.js | 建议 22 或更新版，使用内置测试运行器 |
| Python | 3.9 及以上，发布和验收工具只用标准库 |

在 Android Studio 打开仓库根目录，也可以用命令行。新环境先安装 Android SDK，设置 `ANDROID_HOME` 或在本机写入 `local.properties` 的 `sdk.dir`。首次构建需要下载依赖。

```sh
./gradlew :core:test :app:assembleDebug :app:lintDebug
node --test tools/*.test.mjs
python3 -m unittest discover -s tools -p 'test_*.py'
```

Windows 使用 `gradlew.bat`。已有私有工具链的工作区还可以使用 `./build-local.sh --offline`，该脚本依赖未提交的 `.toolchain/` 目录。日常开发以标准 Wrapper 为准。Android 的 JSON 实现由系统提供，JVM 的 `org.json` 依赖只用于编译与测试。

## 数据流

```mermaid
flowchart LR
  Keys[遥控器] --> Host[MainActivity]
  Host --> Cursor[GuideCursor · ChannelNumber]
  Host --> Guide[ProgramGuideManager]
  Guide -->|后台请求| Repo[ProgramGuideRepository]
  Repo -->|浙江或央视| EPG[节目单]
  Guide -->|主线程更新| Views[GuideView · TransportView · TuneCover]
  Cursor -->|选台或选节目| Tune[Tune]
  Tune --> Player[WebPlayer]
  Player <--> Adapter[player.js]
  Adapter <--> Page[官方网页播放器]
  Player --> Guard[PlaybackWatchdog]
  Guard --> Host
  Host --> Views
```

### 频道与节目单

[Channel](../core/src/main/java/tv/ztv/core/Channel.java) 是唯一的频道目录。序号从 1 开始，业务标识采用网站 ID。新增频道时检查网页路径、节目单 ID、数字键范围、分组数量和[台号表](REMOTE.md)。特殊 ID 如 `cctv5plus`、`cctvjilu` 与 `cctvchild` 不能按屏幕数字推算。

[ProgramGuideRepository](../core/src/main/java/tv/ztv/core/ProgramGuideRepository.java) 读取两组公开节目数据。浙江摘要用 `station_code` 关联频道，日程的 `play_time` 和 `duration` 单位为毫秒。央视同一日期的多个频道合并为一个请求，[CctvSchedule](../core/src/main/java/tv/ztv/core/CctvSchedule.java) 把秒换算为毫秒并隔离缺失或损坏的频道。核对内容时可对照[浙江直播页](https://www.cztv.com/liveTV/106)与[央视节目单](https://tv.cctv.com/epg/)。

[ProgramGuide](../core/src/main/java/tv/ztv/core/ProgramGuide.java) 在工作线程按北京时间过滤、排序、去重，预计算结束时间。区间含开始、不含结束。结束时间缺失时用下一档开始或午夜补全。已知空档不会冒充前一档仍在播放。找当前行和下次切换时间用二分查找。每天 1,440 个分钟标签共享缓存。

[ProgramGuideManager](../core/src/main/java/tv/ztv/core/ProgramGuideManager.java) 只在 UI 调度器修改状态。请求的网络与解析工作交给后台执行器。播出时刻取系统时间，节流和重试取单调时钟。

| 数据 | 更新策略 |
| --- | --- |
| 浙江当前节目摘要 | 约每分钟检查，过期两分钟后不再使用 |
| 当天节目单 | 当前播放和正在浏览的频道约每五分钟检查，央视一次覆盖整组 |
| 央视历史日期 | 浏览时按需获取，成功后保存在当日进程缓存，支持手动更新 |
| 网络失败 | 保留同日有效数据，30 秒后可重试。手动刷新最小间隔 2 秒 |
| 画面时效 | 下个节目边界、北京时间午夜或最多 15 秒后更新。切到后台停止 UI 定时任务 |

切换日期会令旧请求失效。即使电视时钟先向前跳一天再校正，旧回调也无法写回新缓存。网络没有返回时可继续浏览已缓存的频道。

### 播放与恢复

1. [MainActivity](../app/src/main/java/com/example/cztvtv/MainActivity.java) 先呈现原生封面。连续换台合并 150 毫秒内的输入，回看连续跳转合并 240 毫秒内的输入。数字键由 [ChannelNumber](../core/src/main/java/tv/ztv/core/ChannelNumber.java) 处理。
2. [Tune](../core/src/main/java/tv/ztv/core/Tune.java) 表示所选直播或回看。仅当央视节目已结束且开始时间落在今天及前六个北京时间自然日内，才生成官网回看页面。浙江选中节目仍然进入直播。
3. [WebPlayer](../app/src/main/java/com/example/cztvtv/WebPlayer.java) 持有一个前台 WebView，限制主页面的 HTTPS 主机、路径与回看参数。没有通用 JavaScript 到原生代码的桥。网页自己处理播放授权与媒体传输。
4. [player.js](../app/src/main/assets/player.js) 在渲染器内复核当前页面，收起浏览器海报与控件，等待视频帧回调。缺少视频帧 API 时检查媒体就绪状态并等待两次动画帧。向宿主返回有大小上限的状态、时钟、分辨率及画质选项。
5. 央视切台和回看优先沿用已加载的页面控件。开始切换后必须等待新媒体事件或新视频元素，丢弃旧帧。首帧还要匹配频道、直播或回看状态，以及回看日期和时钟。页面控件缺失或超时，回到官方页面导航。复用和重载共享一次启动期限。
6. [PlaybackWatchdog](../core/src/main/java/tv/ztv/core/PlaybackWatchdog.java) 有独立计时器，即使网页不回调也能结束等待。启动最长约 24 秒。播放时间停滞约 5 秒显示缓冲，约 14 秒触发一次恢复，连续正常播放 60 秒后可再次恢复。主动暂停时挂起停滞检查，并拦住网页延迟发出的播放事件。暂停不会修改网页的音量偏好。央视网页可能在控件初始化后重新加载静音偏好，播放适配器只在确认视频正在播放时恢复网页声音，系统音量仍由遥控器控制。
7. [ProgramAvailability](../core/src/main/java/tv/ztv/core/ProgramAvailability.java) 分开记录直播与回看限制。直播受限只关联当前时段，进入下一档后允许重新尝试。从受限节目切走时，旧提示可能仍在页面上。若 1.5 秒后仍无法分辨提示属于哪一档，应用会打开新节目的官网页面独立核对。应用退到后台会取消播放任务，移除并销毁 WebView。重新打开会创建新的播放页面。

### 遥控器与界面

[GuideCursor](../core/src/main/java/tv/ztv/core/GuideCursor.java) 管理分组、频道、节目、刷新、日期与日期列表之间的移动。手动浏览后以开始时间和标题保存选择。刷新后原节目消失时返回合理的当天位置，避免误开别的回看节目。

[ViewingStage](../app/src/main/java/com/example/cztvtv/ViewingStage.java) 将同一个播放区域缩放到预览窗口。节目菜单用 [GuideView](../app/src/main/java/com/example/cztvtv/GuideView.java) 绘制两列各五行，控制栏与画质列表共用 [TransportView](../app/src/main/java/com/example/cztvtv/TransportView.java)。控件沿用原生键盘焦点和选中事件，单个画布不会为每个节目标记独立的 Android View。布局与动效见[界面规范](UI_DESIGN.md)。

## 验证与维护

- 纯 JVM 测试覆盖节目时间、频道、日期切换、焦点边界、数字键、回看、画质与看门狗。节点和事件替身测试覆盖页面变动、旧帧、切换和错误。Python 测试验证测试工具与交付检查。
- [Android TV 工作流](../.github/workflows/android.yml) 以只读仓库权限构建全部变体，保留测试与 Lint 报告七天。签名只在维护者本机完成。
- 页面结构发生变化时，先核对官网实际行为，再调整适配器和测试。请勿把完整网页、播放地址、会话凭据或带个人信息的日志加入仓库。
- 目录与协作入口参考了 [Jellyfin for Android TV](https://github.com/jellyfin/jellyfin-androidtv) 和 [Now in Android](https://github.com/android/nowinandroid) 的组织方式。本项目只有应用和领域逻辑两个构建模块。

[首页](../README.md) · [性能与复现](PERFORMANCE.md) · [发布](RELEASE.md) · [贡献](../CONTRIBUTING.md)
